pipeline {
    agent any

    options {
        timestamps()
        disableConcurrentBuilds()
        buildDiscarder(logRotator(numToKeepStr: '10'))
    }

    environment {
        CI = 'true'
    }

    stages {
        stage('Checkout') {
            steps {
                checkout scm
            }
        }

        stage('Backend Maven Tests') {
            steps {
                sh '''
                    chmod +x mvnw
                    ./mvnw -B verify
                '''
            }
            post {
                always {
                    junit allowEmptyResults: true, testResults: '**/target/surefire-reports/*.xml'
                    archiveArtifacts artifacts: '**/target/site/jacoco/jacoco.xml', allowEmptyArchive: true
                }
            }
        }

        stage('Python ML Worker Tests') {
            steps {
                dir('yield-ml-worker') {
                    sh '''
                        ruff check .
                        pytest --ignore=tests/test_ml_pipeline.py --cov=. --cov-report=xml:coverage.xml --cov-report=term-missing
                    '''
                }
            }
            post {
                always {
                    archiveArtifacts artifacts: 'yield-ml-worker/coverage.xml', allowEmptyArchive: true
                }
            }
        }

        stage('Frontend Angular Tests & Build') {
            steps {
                sh '''
                    npm --prefix frontend ci
                    npm --prefix frontend run test:ci
                    test -f frontend/coverage/olivesmart-frontend/lcov.info
                    sed -i 's|\\\\|/|g; s|^SF:src/|SF:frontend/src/|' frontend/coverage/olivesmart-frontend/lcov.info
                    npm --prefix frontend run build -- --configuration production
                '''
            }
            post {
                always {
                    archiveArtifacts artifacts: 'frontend/coverage/olivesmart-frontend/lcov.info', allowEmptyArchive: true
                }
            }
        }

        stage('SonarQube Cloud Scan') {
            steps {
                withCredentials([string(credentialsId: 'SONAR_TOKEN', variable: 'SONAR_TOKEN')]) {
                    sh '''
                        sonar-scanner \
                            -Dsonar.host.url=https://sonarcloud.io \
                            -Dsonar.token="${SONAR_TOKEN}" \
                            -Dsonar.java.libraries="$HOME/.m2/repository/**/*.jar" \
                            -Dsonar.java.test.libraries="$HOME/.m2/repository/**/*.jar" \
                            -Dsonar.qualitygate.wait=true
                    '''
                }
            }
        }

        stage('Validate Docker Compose Config') {
            steps {
                sh 'docker compose config -q'
            }
        }
    }

    post {
        always {
            cleanWs(deleteDirs: true, notFailBuild: true)
        }
    }
}
